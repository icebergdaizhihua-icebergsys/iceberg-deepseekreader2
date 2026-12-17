package org.icebergarcheology.deepseekarchive.importer

import android.util.JsonReader
import android.util.JsonToken
import org.icebergarcheology.deepseekarchive.model.ParsedConversation
import org.icebergarcheology.deepseekarchive.parser.ConversationParser
import java.io.InputStream
import java.io.InputStreamReader

object JsonStreamParser {
    fun parse(
        input: InputStream,
        onConversation: (ParsedConversation) -> Unit,
        onParsedObject: () -> Unit = {},
    ): Int {
        var count = 0
        JsonReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
            reader.isLenient = false
            fun emitPayload(payload: Any?) {
                when (payload) {
                    is List<*> -> payload.forEach(::emitPayload)
                    is Map<*, *> -> {
                        val structural = listOf("mapping", "messages", "chat_messages", "turns", "parts", "items")
                        if (structural.any { payload.containsKey(it) }) {
                            onParsedObject()
                            ConversationParser.normalize(payload)?.let {
                                onConversation(it)
                                count++
                            }
                        } else {
                            var foundContainer = false
                            for (key in listOf(
                                "conversations", "chats", "chat_sessions", "sessions",
                                "items", "data", "result", "history", "records",
                            )) {
                                val value = payload[key]
                                if (value is List<*> || value is Map<*, *>) {
                                    emitPayload(value)
                                    foundContainer = true
                                    break
                                }
                            }
                            if (!foundContainer) {
                                onParsedObject()
                                ConversationParser.normalize(payload)?.let {
                                    onConversation(it)
                                    count++
                                }
                            }
                        }
                    }
                }
            }

            fun readValue(): Any? {
                return when (reader.peek()) {
                    JsonToken.BEGIN_OBJECT -> {
                        val map = LinkedHashMap<String, Any?>()
                        reader.beginObject()
                        while (reader.hasNext()) {
                            val name = reader.nextName()
                            map[name] = readValue()
                        }
                        reader.endObject()
                        map
                    }
                    JsonToken.BEGIN_ARRAY -> {
                        val list = ArrayList<Any?>()
                        reader.beginArray()
                        while (reader.hasNext()) list.add(readValue())
                        reader.endArray()
                        list
                    }
                    JsonToken.STRING -> reader.nextString()
                    JsonToken.NUMBER -> {
                        val raw = reader.nextString()
                        if (raw.contains('.') || raw.contains('e', true)) raw.toDoubleOrNull() ?: 0.0
                        else raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: 0.0
                    }
                    JsonToken.BOOLEAN -> reader.nextBoolean()
                    JsonToken.NULL -> {
                        reader.nextNull()
                        null
                    }
                    JsonToken.END_DOCUMENT, JsonToken.END_ARRAY, JsonToken.END_OBJECT, JsonToken.NAME -> null
                }
            }

            when (reader.peek()) {
                JsonToken.BEGIN_ARRAY -> {
                    // True streaming for the official top-level `[ conversation, ... ]`
                    // export: one conversation object is alive at a time.
                    reader.beginArray()
                    while (reader.hasNext()) {
                        val value = readValue()
                        emitPayload(value)
                    }
                    reader.endArray()
                }
                JsonToken.BEGIN_OBJECT -> emitPayload(readValue())
                JsonToken.END_DOCUMENT -> return 0
                else -> {
                    emitPayload(readValue())
                }
            }
        }
        return count
    }
}

