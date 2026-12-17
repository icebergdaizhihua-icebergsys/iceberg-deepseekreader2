package org.icebergarcheology.deepseekarchive.importer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import org.icebergarcheology.deepseekarchive.model.AccountProfile
import org.icebergarcheology.deepseekarchive.parser.TextTokens
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

data class AccountSource(
    val profile: AccountProfile,
    val conversationUri: Uri,
    val label: String,
    val sourceBytes: Long,
    val sessionUris: List<Uri> = emptyList(),
    val attachmentUris: Map<String, String> = emptyMap(),
)

object SafSourceDiscovery {
    fun discoverTree(context: Context, treeUri: Uri): List<AccountSource> {
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalArgumentException("无法打开所选文件夹，请重新授权。")
        if (!root.exists() || !root.isDirectory) throw IllegalArgumentException("所选 URI 不是可读取的文件夹。")

        val direct = findChild(root, "conversations.json")
        if (direct != null) return listOf(sourceFromDirectory(context, root, direct))

        if (root.name.equals("chat_sessions", ignoreCase = true)) {
            val sessions = sessionFiles(root)
            if (sessions.isNotEmpty()) {
                return listOf(sourceFromChatSessions(context, root, sessions, null))
            }
        }
        val rootChatSessions = findDirectory(root, "chat_sessions")
        if (rootChatSessions != null) {
            val sessions = sessionFiles(rootChatSessions)
            if (sessions.isNotEmpty()) {
                return listOf(sourceFromChatSessions(context, rootChatSessions, sessions, root))
            }
        }

        val foundOld = mutableListOf<Pair<DocumentFile, DocumentFile>>()
        val foundNew = mutableListOf<Pair<DocumentFile, Pair<DocumentFile, List<DocumentFile>>>>()
        fun walk(directory: DocumentFile, depth: Int) {
            if (depth > 3) return
            val children = try {
                directory.listFiles()
            } catch (_: SecurityException) {
                emptyArray()
            }
            val conversation = children.firstOrNull { it.isFile && it.name.equals("conversations.json", ignoreCase = true) }
            if (conversation != null) {
                foundOld += directory to conversation
                return
            }
            val chatSessions = children.firstOrNull { it.isDirectory && it.name.equals("chat_sessions", ignoreCase = true) }
            if (chatSessions != null) {
                val sessions = sessionFiles(chatSessions)
                if (sessions.isNotEmpty()) {
                    foundNew += directory to (chatSessions to sessions)
                    return
                }
            }
            if (directory.name.equals("chat_sessions", ignoreCase = true)) {
                val sessions = sessionFiles(directory)
                if (sessions.isNotEmpty()) {
                    foundNew += directory to (directory to sessions)
                    return
                }
                return
            }
            children.filter { it.isDirectory && !it.name.orEmpty().startsWith(".") }
                .forEach { walk(it, depth + 1) }
        }
        walk(root, 0)
        if (foundOld.isEmpty() && foundNew.isEmpty()) {
            throw IllegalArgumentException("文件夹中没有找到 conversations.json 或 chat_sessions。请选择 DeepSeek 导出文件夹。")
        }
        val result = mutableListOf<AccountSource>()
        foundOld.forEach { (directory, conversation) ->
            result += sourceFromDirectory(context, directory, conversation)
        }
        foundNew.forEach { (directory, pair) ->
            val (chatSessions, sessions) = pair
            val accountRoot = if (directory.name.equals("chat_sessions", ignoreCase = true) &&
                directory.uri == chatSessions.uri
            ) null else directory
            result += sourceFromChatSessions(context, chatSessions, sessions, accountRoot)
        }
        return result.sortedWith(
            compareBy<AccountSource> { it.profile.folderName.lowercase(Locale.ROOT) }
                .thenBy { it.label }
        )
    }

    fun discoverSingleFile(context: Context, uri: Uri): AccountSource {
        val document = DocumentFile.fromSingleUri(context, uri)
        val name = displayName(context, uri) ?: document?.name ?: "conversations.json"
        val folder = name.substringBeforeLast('.', name)
        val hash = sha1(uri.toString()).take(20)
        return AccountSource(
            profile = AccountProfile(
                uid = "uri:$hash",
                displayName = folder.ifBlank { "JSON 文件" },
                folderName = folder,
                snapshotLabel = name,
            ),
            conversationUri = uri,
            label = name,
            sourceBytes = sizeOf(context, uri),
        )
    }

    fun fileSize(context: Context, uri: Uri): Long = sizeOf(context, uri)

    private fun sourceFromDirectory(context: Context, directory: DocumentFile, conversation: DocumentFile): AccountSource {
        val user = findChild(directory, "user.json")?.let { readProfileFile(context, it.uri) }
        val folderName = directory.name.orEmpty().ifBlank { "DeepSeek 导出" }
        val fallbackUid = "tree:" + sha1(directory.uri.toString()).take(20)
        val profile = profileFromJson(user, folderName, fallbackUid)
        return AccountSource(
            profile = profile,
            conversationUri = conversation.uri,
            label = conversation.name ?: "conversations.json",
            sourceBytes = sizeOf(context, conversation.uri),
        )
    }

    private fun sourceFromChatSessions(
        context: Context,
        chatSessions: DocumentFile,
        sessions: List<DocumentFile>,
        accountRoot: DocumentFile?,
    ): AccountSource {
        val userDocument = accountRoot?.let { findChild(it, "user.json") }
        val user = userDocument?.let { readProfileFile(context, it.uri) }
        val folderName = accountRoot?.name.orEmpty().ifBlank {
            deriveExportFolderName(chatSessions) ?: "DeepSeek 导出"
        }
        val fallbackUid = "tree:" + sha1((accountRoot?.uri ?: chatSessions.uri).toString()).take(20)
        val profile = profileFromJson(user, folderName, fallbackUid)
        val attachmentUris = collectAttachmentUris(chatSessions)
        val sessionUris = sessions.map { it.uri }
        val bytes = sessions.sumOf { document ->
            document.length().takeIf { it > 0L } ?: sizeOf(context, document.uri)
        }
        return AccountSource(
            profile = profile,
            conversationUri = chatSessions.uri,
            label = "chat_sessions · ${sessions.size} 个会话",
            sourceBytes = bytes,
            sessionUris = sessionUris,
            attachmentUris = attachmentUris,
        )
    }

    private fun collectAttachmentUris(chatSessions: DocumentFile): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val directories = try {
            chatSessions.listFiles()
        } catch (_: SecurityException) {
            emptyArray()
        }
        directories.filter { it.isDirectory && it.name.orEmpty().endsWith("_files", ignoreCase = true) }
            .forEach { directory ->
                val files = try {
                    directory.listFiles()
                } catch (_: SecurityException) {
                    emptyArray()
                }
                files.filter { it.isFile }.forEach { file ->
                    val name = file.name ?: return@forEach
                    val dirName = directory.name ?: return@forEach
                    val uri = file.uri.toString()
                    result["chat_sessions/$dirName/$name"] = uri
                    result["$dirName/$name"] = uri
                }
            }
        return result
    }

    private fun deriveExportFolderName(chatSessions: DocumentFile): String? {
        val path = chatSessions.uri.path ?: return null
        val decoded = Uri.decode(path).trimEnd('/')
        val parts = decoded.split('/')
        val index = parts.indexOfLast { it.equals("chat_sessions", ignoreCase = true) }
        return if (index > 0) parts[index - 1].substringAfter(':') else null
    }

    private fun sessionFiles(directory: DocumentFile): List<DocumentFile> {
        val children = try {
            directory.listFiles()
        } catch (_: SecurityException) {
            emptyArray()
        }
        return children.filter { child ->
            child.isFile &&
                child.name.orEmpty().endsWith(".json", ignoreCase = true) &&
                !child.name.equals("chat_session_index.json", ignoreCase = true)
        }.sortedBy { it.name.orEmpty().lowercase(Locale.ROOT) }
    }

    private fun findChild(directory: DocumentFile, name: String): DocumentFile? =
        try {
            directory.listFiles().firstOrNull { it.isFile && it.name.equals(name, ignoreCase = true) }
        } catch (_: SecurityException) {
            null
        }

    private fun findDirectory(directory: DocumentFile, name: String): DocumentFile? =
        try {
            directory.listFiles().firstOrNull { it.isDirectory && it.name.equals(name, ignoreCase = true) }
        } catch (_: SecurityException) {
            null
        }

    private fun readProfileFile(context: Context, uri: Uri): JSONObject? {
        return try {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                val text = reader.readText()
                if (text.length > 2_000_000) null else JSONObject(text)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun profileFromJson(raw: JSONObject?, folderName: String, fallbackUid: String): AccountProfile {
        val obj = raw ?: JSONObject()
        val data = obj.optJSONObject("data")
        val root = data?.takeIf { it.has("user_id") || it.has("oauth_profiles") || it.has("mobile") }
            ?: obj.optJSONObject("user")
            ?: obj
        val uid = root.optString("user_id").ifBlank { root.optString("id") }.ifBlank { root.optString("uid") }
            .ifBlank { fallbackUid }
        val email = root.optString("email").takeIf { it.isNotBlank() && it != "null" }
        val mobileObject = root.optJSONObject("mobile")
        val mobile = if (mobileObject != null) {
            (mobileObject.optString("area_code").trim() + " " + mobileObject.optString("mobile_number").trim()).trim()
        } else {
            root.optString("mobile").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
        }
        var provider: String? = null
        var displayName = ""
        val profiles = root.optJSONArray("oauth_profiles")
        if (profiles != null) {
            for (index in 0 until profiles.length()) {
                val item = profiles.optJSONObject(index) ?: continue
                provider = item.optString("provider").lowercase(Locale.ROOT)
                    .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
                    .takeIf { it.isNotBlank() } ?: provider
                val profileValue = item.opt("profile_json") ?: item.optJSONObject("profile")
                val profileObject = when (profileValue) {
                    is JSONObject -> profileValue
                    is String -> try {
                        JSONObject(profileValue)
                    } catch (_: Exception) {
                        null
                    }
                    else -> null
                }
                displayName = profileObject?.optString("name")?.trim().orEmpty()
                if (displayName.isNotEmpty()) break
            }
        }
        if (displayName.isEmpty()) {
            displayName = root.optString("nickname").ifBlank { root.optString("name") }
                .ifBlank { root.optString("display_name") }.ifBlank { email.orEmpty() }
                .ifBlank { TextTokens.maskMobile(mobile) }
        }
        if (displayName.isBlank()) displayName = "DeepSeek 账号 ${uid.takeLast(6)}"
        val snapshot = Regex("^deepseek_data[-_ ]*", RegexOption.IGNORE_CASE).replace(folderName, "快照 ")
        return AccountProfile(
            uid = uid,
            displayName = displayName,
            folderName = folderName,
            snapshotLabel = snapshot,
            email = email,
            mobile = mobile.takeIf { it.isNotBlank() },
            provider = provider,
        )
    }

    private fun displayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun sizeOf(context: Context, uri: Uri): Long {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0).coerceAtLeast(0L) else 0L
            } ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    private fun sha1(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

