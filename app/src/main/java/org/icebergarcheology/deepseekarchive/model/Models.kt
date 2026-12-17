package org.icebergarcheology.deepseekarchive.model

data class AccountProfile(
    val uid: String,
    val displayName: String,
    val folderName: String,
    val snapshotLabel: String,
    val email: String? = null,
    val mobile: String? = null,
    val provider: String? = null,
)

data class ParsedMessage(
    val seq: Int,
    val extId: String,
    val parentId: String?,
    val role: String,
    val content: String,
    val thinking: String,
    val model: String?,
    val createdTs: Double?,
    val filesJson: String,
    val extrasJson: String,
)

data class ParsedConversation(
    val extId: String,
    val title: String,
    val createdTs: Double?,
    val updatedTs: Double?,
    val model: String?,
    val messages: List<ParsedMessage>,
    val rawHash: String,
)

data class AccountInfo(
    val id: Long,
    val uid: String,
    val displayName: String,
    val folderName: String,
    val snapshotLabel: String,
    val mobile: String?,
    val email: String?,
    val provider: String?,
    val conversationCount: Int,
    val messageCount: Int,
)

data class ArchiveStats(
    val accounts: Int = 0,
    val conversations: Int = 0,
    val messages: Long = 0L,
    val dbBytes: Long = 0,
    val walBytes: Long = 0,
    val shmBytes: Long = 0,
    val totalBytes: Long = 0,
)

data class ConversationSummary(
    val id: Long,
    val accountId: Long,
    val extId: String,
    val title: String,
    val updatedTs: Double?,
    val model: String?,
    val messageCount: Int,
    val isFavorite: Boolean,
    val isRead: Boolean,
)

data class MessageView(
    val id: Long,
    val conversationId: Long,
    val seq: Int,
    val role: String,
    val content: String,
    val thinking: String,
    val model: String?,
    val createdTs: Double?,
    val filesJson: String,
    val extrasJson: String,
)

data class SearchHit(
    val messageId: Long,
    val conversationId: Long,
    val accountId: Long,
    val seq: Int,
    val role: String,
    val conversationTitle: String,
    val snippet: String,
    val createdTs: Double?,
    val model: String?,
    val hasThinking: Boolean,
)

data class SearchResponse(
    val query: String = "",
    val hits: List<SearchHit> = emptyList(),
    val hasMore: Boolean = false,
    val elapsedMs: Double = 0.0,
    val error: String? = null,
)

enum class ImportPhase {
    IDLE,
    RUNNING,
    DONE,
    CANCELLED,
    ERROR,
}

data class ImportState(
    val phase: ImportPhase = ImportPhase.IDLE,
    val message: String = "尚未导入",
    val sourceIndex: Int = 0,
    val sourceTotal: Int = 0,
    val currentName: String = "",
    val imported: Int = 0,
    val updated: Int = 0,
    val skipped: Int = 0,
    val messages: Long = 0,
    val sourceBytes: Long = 0,
    val elapsedMs: Long = 0,
    val peakPssMb: Double = 0.0,
    val error: String? = null,
)

data class DbInfo(
    val sqliteVersion: String,
    val fts5Available: Boolean,
)

