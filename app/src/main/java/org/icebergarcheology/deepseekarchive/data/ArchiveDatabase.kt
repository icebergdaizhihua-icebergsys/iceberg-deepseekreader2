package org.icebergarcheology.deepseekarchive.data

import android.content.Context
import android.database.Cursor
import io.requery.android.database.sqlite.SQLiteDatabase
import io.requery.android.database.sqlite.SQLiteStatement
import org.icebergarcheology.deepseekarchive.model.AccountInfo
import org.icebergarcheology.deepseekarchive.model.AccountProfile
import org.icebergarcheology.deepseekarchive.model.ArchiveStats
import org.icebergarcheology.deepseekarchive.model.ConversationSummary
import org.icebergarcheology.deepseekarchive.model.DbInfo
import org.icebergarcheology.deepseekarchive.model.MessageView
import org.icebergarcheology.deepseekarchive.model.ParsedConversation
import org.icebergarcheology.deepseekarchive.model.SearchHit
import org.icebergarcheology.deepseekarchive.model.SearchResponse
import org.icebergarcheology.deepseekarchive.parser.TextTokens
import java.io.File
import java.util.Locale

class ArchiveDatabase(context: Context) {
    private val appContext = context.applicationContext
    val directory: File = File(appContext.filesDir, "archive").also { it.mkdirs() }
    val dbFile: File = File(directory, "archive.db")
    private var db: SQLiteDatabase = openDatabase()

    private fun openDatabase(): SQLiteDatabase {
        val wasNew = !dbFile.exists()
        val database = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        database.rawQuery("PRAGMA busy_timeout=15000", null).use { it.moveToFirst() }
        database.rawQuery("PRAGMA temp_store=MEMORY", null).use { it.moveToFirst() }
        database.rawQuery("PRAGMA cache_size=-32768", null).use { it.moveToFirst() }
        database.rawQuery("PRAGMA synchronous=NORMAL", null).use { it.moveToFirst() }
        try {
            database.rawQuery("PRAGMA journal_mode=WAL", null).use { it.moveToFirst() }
        } catch (_: Exception) {
        }
        if (wasNew || database.version == 0) {
            try {
                database.rawQuery("PRAGMA auto_vacuum=INCREMENTAL", null).use { it.moveToFirst() }
                database.execSQL("VACUUM")
            } catch (_: Exception) {
            }
            createSchema(database)
            database.version = SCHEMA_VERSION
        }
        return database
    }

    private fun createSchema(database: SQLiteDatabase) {
        val statements = listOf(
            """
            CREATE TABLE IF NOT EXISTS meta (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS accounts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                uid TEXT NOT NULL UNIQUE,
                display_name TEXT NOT NULL,
                custom_name TEXT,
                folder_name TEXT,
                email TEXT,
                mobile TEXT,
                provider TEXT,
                avatar_url TEXT,
                snapshot_label TEXT,
                created_at REAL NOT NULL,
                last_import_at REAL
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS conversations (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                account_id INTEGER NOT NULL,
                ext_id TEXT NOT NULL,
                title TEXT NOT NULL,
                created_ts REAL,
                updated_ts REAL,
                model TEXT,
                raw_hash TEXT NOT NULL,
                source_file TEXT,
                imported_at REAL NOT NULL,
                is_favorite INTEGER NOT NULL DEFAULT 0,
                is_read INTEGER NOT NULL DEFAULT 0,
                tags TEXT NOT NULL DEFAULT '',
                UNIQUE(account_id, ext_id)
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                conversation_id INTEGER NOT NULL,
                account_id INTEGER NOT NULL,
                seq INTEGER NOT NULL,
                ext_id TEXT,
                parent_id TEXT,
                role TEXT NOT NULL,
                content TEXT NOT NULL DEFAULT '',
                thinking TEXT NOT NULL DEFAULT '',
                cjk TEXT NOT NULL DEFAULT '',
                lex TEXT NOT NULL DEFAULT '',
                model TEXT,
                created_ts REAL,
                files_json TEXT NOT NULL DEFAULT '[]',
                extras_json TEXT NOT NULL DEFAULT '[]',
                UNIQUE(conversation_id, seq)
            )
            """,
            "CREATE INDEX IF NOT EXISTS idx_conversations_account_updated ON conversations(account_id, updated_ts DESC)",
            "CREATE INDEX IF NOT EXISTS idx_conversations_updated ON conversations(updated_ts DESC)",
            "CREATE INDEX IF NOT EXISTS idx_messages_conversation_seq ON messages(conversation_id, seq)",
            "CREATE INDEX IF NOT EXISTS idx_messages_account_role ON messages(account_id, role, created_ts)",
            "CREATE INDEX IF NOT EXISTS idx_messages_created ON messages(created_ts DESC)",
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS messages_fts USING fts5(
                content UNINDEXED,
                thinking UNINDEXED,
                cjk,
                lex,
                content='messages',
                content_rowid='id',
                tokenize='unicode61 remove_diacritics 0'
            )
            """,
            """
            CREATE TRIGGER IF NOT EXISTS messages_ai AFTER INSERT ON messages BEGIN
                INSERT INTO messages_fts(rowid, content, thinking, cjk, lex)
                VALUES (new.id, new.content, new.thinking, new.cjk, new.lex);
            END
            """,
            """
            CREATE TRIGGER IF NOT EXISTS messages_ad AFTER DELETE ON messages BEGIN
                INSERT INTO messages_fts(messages_fts, rowid, content, thinking, cjk, lex)
                VALUES ('delete', old.id, old.content, old.thinking, old.cjk, old.lex);
            END
            """,
            """
            CREATE TRIGGER IF NOT EXISTS messages_au AFTER UPDATE OF content, thinking, cjk, lex ON messages BEGIN
                INSERT INTO messages_fts(messages_fts, rowid, content, thinking, cjk, lex)
                VALUES ('delete', old.id, old.content, old.thinking, old.cjk, old.lex);
                INSERT INTO messages_fts(rowid, content, thinking, cjk, lex)
                VALUES (new.id, new.content, new.thinking, new.cjk, new.lex);
            END
            """,
        )
        statements.forEach(database::execSQL)
    }

    fun upsertAccount(profile: AccountProfile, now: Double = System.currentTimeMillis() / 1000.0): Long {
        val existing = db.rawQuery("SELECT id FROM accounts WHERE uid=?", arrayOf(profile.uid)).use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else null
        }
        if (existing != null) {
            db.execSQL(
                """
                UPDATE accounts SET display_name=?, folder_name=?, email=COALESCE(?, email),
                    mobile=COALESCE(?, mobile), provider=COALESCE(?, provider),
                    snapshot_label=?, last_import_at=? WHERE id=?
                """.trimIndent(),
                arrayOf<Any?>(
                    profile.displayName,
                    profile.folderName,
                    profile.email,
                    profile.mobile,
                    profile.provider,
                    profile.snapshotLabel,
                    now,
                    existing,
                ),
            )
            return existing
        }
        val statement = db.compileStatement(
            """
            INSERT INTO accounts(uid, display_name, folder_name, email, mobile, provider,
                snapshot_label, created_at, last_import_at)
            VALUES(?,?,?,?,?,?,?,?,?)
            """.trimIndent()
        )
        statement.use { st ->
            st.bindString(1, profile.uid)
            st.bindString(2, profile.displayName)
            bindNullableString(st, 3, profile.folderName)
            bindNullableString(st, 4, profile.email)
            bindNullableString(st, 5, profile.mobile)
            bindNullableString(st, 6, profile.provider)
            bindNullableString(st, 7, profile.snapshotLabel)
            st.bindDouble(8, now)
            st.bindDouble(9, now)
            return st.executeInsert()
        }
    }

    inner class ImportWriter(val accountId: Long) : AutoCloseable {
        private var inTransaction = false
        private var pending = 0
        var imported = 0
            private set
        var updated = 0
            private set
        var skipped = 0
            private set
        var messageCount = 0L
            private set

        private val insertConversation: SQLiteStatement = db.compileStatement(
            """
            INSERT INTO conversations(account_id, ext_id, title, created_ts, updated_ts,
                model, raw_hash, source_file, imported_at)
            VALUES(?,?,?,?,?,?,?,?,?)
            """.trimIndent()
        )
        private val insertMessage: SQLiteStatement = db.compileStatement(
            """
            INSERT INTO messages(conversation_id, account_id, seq, ext_id, parent_id, role,
                content, thinking, cjk, lex, model, created_ts, files_json, extras_json)
            VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """.trimIndent()
        )

        private fun ensureTransaction() {
            if (!inTransaction) {
                db.beginTransactionNonExclusive()
                inTransaction = true
            }
        }

        fun write(conversation: ParsedConversation, sourceLabel: String, now: Double): String {
            val existing = db.rawQuery(
                "SELECT id, raw_hash, updated_ts FROM conversations WHERE account_id=? AND ext_id=?",
                arrayOf<Any?>(accountId, conversation.extId),
            ).use { cursor ->
                if (!cursor.moveToFirst()) null
                else Triple(cursor.getLong(0), cursor.getString(1), cursor.getDoubleOrNull(2))
            }
            if (existing != null && existing.second == conversation.rawHash) {
                skipped++
                return "skipped"
            }
            if (existing != null && existing.third != null && conversation.updatedTs != null &&
                existing.third!! > conversation.updatedTs + 0.001
            ) {
                skipped++
                return "skipped"
            }
            ensureTransaction()
            val convId: Long
            val outcome: String
            if (existing != null) {
                convId = existing.first
                db.execSQL("DELETE FROM messages WHERE conversation_id=?", arrayOf(convId))
                db.execSQL(
                    """
                    UPDATE conversations SET title=?, created_ts=?, updated_ts=?, model=?,
                        raw_hash=?, source_file=?, imported_at=? WHERE id=?
                    """.trimIndent(),
                    arrayOf<Any?>(
                        conversation.title,
                        conversation.createdTs,
                        conversation.updatedTs,
                        conversation.model,
                        conversation.rawHash,
                        sourceLabel,
                        now,
                        convId,
                    ),
                )
                updated++
                outcome = "updated"
            } else {
                insertConversation.clearBindings()
                insertConversation.bindLong(1, accountId)
                insertConversation.bindString(2, conversation.extId)
                insertConversation.bindString(3, conversation.title)
                bindNullableDouble(insertConversation, 4, conversation.createdTs)
                bindNullableDouble(insertConversation, 5, conversation.updatedTs)
                bindNullableString(insertConversation, 6, conversation.model)
                insertConversation.bindString(7, conversation.rawHash)
                insertConversation.bindString(8, sourceLabel)
                insertConversation.bindDouble(9, now)
                convId = insertConversation.executeInsert()
                imported++
                outcome = "imported"
            }

            conversation.messages.forEach { message ->
                val combined = if (message.thinking.isEmpty()) message.content else message.content + " " + message.thinking
                insertMessage.clearBindings()
                insertMessage.bindLong(1, convId)
                insertMessage.bindLong(2, accountId)
                insertMessage.bindLong(3, message.seq.toLong())
                bindNullableString(insertMessage, 4, message.extId)
                bindNullableString(insertMessage, 5, message.parentId)
                insertMessage.bindString(6, message.role)
                insertMessage.bindString(7, message.content)
                insertMessage.bindString(8, message.thinking)
                insertMessage.bindString(9, TextTokens.cjkTokens(combined))
                insertMessage.bindString(10, TextTokens.lexTokens(combined))
                bindNullableString(insertMessage, 11, message.model)
                bindNullableDouble(insertMessage, 12, message.createdTs)
                insertMessage.bindString(13, message.filesJson)
                insertMessage.bindString(14, message.extrasJson)
                insertMessage.executeInsert()
                messageCount++
                pending++
            }
            pending += 1
            if (pending >= 500) commit()
            return outcome
        }

        fun commit() {
            if (inTransaction) {
                db.setTransactionSuccessful()
                db.endTransaction()
                inTransaction = false
            }
            pending = 0
        }

        fun rollback() {
            if (inTransaction) {
                db.endTransaction()
                inTransaction = false
            }
            pending = 0
        }

        override fun close() {
            commit()
            listOf(insertConversation, insertMessage).forEach {
                try {
                    it.close()
                } catch (_: Exception) {
                }
            }
        }
    }

    fun listAccounts(): List<AccountInfo> {
        val sql = """
            SELECT a.id, a.uid, a.custom_name, a.display_name, a.folder_name, a.snapshot_label,
                   a.mobile, a.email, a.provider,
                   (SELECT COUNT(*) FROM conversations c WHERE c.account_id=a.id) AS conversation_count,
                   (SELECT COUNT(*) FROM messages m WHERE m.account_id=a.id) AS message_count
            FROM accounts a ORDER BY a.created_at ASC, a.id ASC
        """.trimIndent()
        return db.rawQuery(sql, null).use { cursor ->
            val result = mutableListOf<AccountInfo>()
            while (cursor.moveToNext()) {
                result += AccountInfo(
                    id = cursor.getLong(0),
                    uid = cursor.getString(1) ?: "",
                    displayName = cursor.getString(2) ?: cursor.getString(3) ?: "账号",
                    folderName = cursor.getString(4) ?: "",
                    snapshotLabel = cursor.getString(5) ?: "",
                    mobile = cursor.getStringOrNull(6),
                    email = cursor.getStringOrNull(7),
                    provider = cursor.getStringOrNull(8),
                    conversationCount = cursor.getInt(9),
                    messageCount = cursor.getInt(10),
                )
            }
            result
        }
    }

    fun archiveStats(): ArchiveStats {
        val accounts = count("SELECT COUNT(*) FROM accounts")
        val conversations = count("SELECT COUNT(*) FROM conversations")
        val messages = count("SELECT COUNT(*) FROM messages").toLong()
        val dbBytes = dbFile.length()
        val walBytes = File(dbFile.path + "-wal").length()
        val shmBytes = File(dbFile.path + "-shm").length()
        val dataBytes = directory.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
        return ArchiveStats(
            accounts = accounts,
            conversations = conversations,
            messages = messages,
            dbBytes = dbBytes,
            walBytes = walBytes,
            shmBytes = shmBytes,
            totalBytes = maxOf(dbBytes + walBytes + shmBytes, dataBytes),
        )
    }

    fun listRecentConversations(limit: Int = 50): List<ConversationSummary> {
        val sql = """
            SELECT c.id, c.account_id, c.ext_id, c.title, c.updated_ts, c.model,
                   (SELECT COUNT(*) FROM messages m WHERE m.conversation_id=c.id) AS message_count,
                   c.is_favorite, c.is_read
            FROM conversations c
            ORDER BY c.updated_ts DESC, c.id DESC
            LIMIT ?
        """.trimIndent()
        return db.rawQuery(sql, arrayOf(limit)).use { cursor ->
            val result = mutableListOf<ConversationSummary>()
            while (cursor.moveToNext()) {
                result += ConversationSummary(
                    id = cursor.getLong(0),
                    accountId = cursor.getLong(1),
                    extId = cursor.getString(2) ?: "",
                    title = cursor.getString(3) ?: "未命名对话",
                    updatedTs = cursor.getDoubleOrNull(4),
                    model = cursor.getStringOrNull(5),
                    messageCount = cursor.getInt(6),
                    isFavorite = cursor.getInt(7) != 0,
                    isRead = cursor.getInt(8) != 0,
                )
            }
            result
        }
    }

    fun search(rawQuery: String, limit: Int = 50): SearchResponse {
        val query = rawQuery.trim()
        if (query.isEmpty()) return SearchResponse()
        val started = System.nanoTime()
        val built = TextTokens.buildFtsQuery(query)
        if (built.error != null || built.expression == null) {
            return SearchResponse(query = query, error = built.error)
        }
        val hits = mutableListOf<SearchHit>()
        val escaped = query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        try {
            db.rawQuery(
                """
                SELECT c.id, c.account_id, c.title, c.updated_ts, c.model, c.is_favorite, c.is_read,
                       (SELECT COUNT(*) FROM messages m WHERE m.conversation_id=c.id) AS message_count
                FROM conversations c
                WHERE lower(c.title) LIKE lower(?) ESCAPE '\'
                ORDER BY c.updated_ts DESC LIMIT 10
                """.trimIndent(),
                arrayOf("%$escaped%"),
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    hits += SearchHit(
                        messageId = -cursor.getLong(0),
                        conversationId = cursor.getLong(0),
                        accountId = cursor.getLong(1),
                        seq = -1,
                        role = "title",
                        conversationTitle = cursor.getString(2) ?: "未命名对话",
                        snippet = "会话标题包含关键词 · ${cursor.getInt(7)} 条消息",
                        createdTs = cursor.getDoubleOrNull(3),
                        model = cursor.getStringOrNull(4),
                        hasThinking = false,
                    )
                }
            }
            val sql = """
                SELECT m.id, m.conversation_id, m.account_id, m.seq, m.role,
                       m.content, m.thinking, m.created_ts, m.model,
                       c.title AS conversation_title,
                       bm25(messages_fts, 0.0, 0.0, 2.5, 3.0) AS score
                FROM messages_fts
                JOIN messages m ON m.id=messages_fts.rowid
                JOIN conversations c ON c.id=m.conversation_id
                WHERE messages_fts MATCH ?
                ORDER BY score ASC, m.created_ts DESC
                LIMIT ?
            """.trimIndent()
            db.rawQuery(sql, arrayOf<Any?>(built.expression, limit + 1)).use { cursor ->
                var messageRows = 0
                while (cursor.moveToNext()) {
                    if (messageRows >= limit) break
                    val content = cursor.getString(5) ?: ""
                    val thinking = cursor.getString(6) ?: ""
                    hits += SearchHit(
                        messageId = cursor.getLong(0),
                        conversationId = cursor.getLong(1),
                        accountId = cursor.getLong(2),
                        seq = cursor.getInt(3),
                        role = cursor.getString(4) ?: "assistant",
                        conversationTitle = cursor.getString(9) ?: "未命名对话",
                        snippet = TextTokens.makeSnippet(content, thinking, built.literals),
                        createdTs = cursor.getDoubleOrNull(7),
                        model = cursor.getStringOrNull(8),
                        hasThinking = thinking.isNotEmpty(),
                    )
                    messageRows++
                }
            }
            val elapsed = (System.nanoTime() - started) / 1_000_000.0
            return SearchResponse(
                query = query,
                hits = hits.take(limit),
                hasMore = hits.size > limit,
                elapsedMs = elapsed,
            )
        } catch (error: Exception) {
            return SearchResponse(
                query = query,
                error = "搜索失败：${error.message ?: error.javaClass.simpleName}",
                elapsedMs = (System.nanoTime() - started) / 1_000_000.0,
            )
        }
    }

    fun conversationTitle(conversationId: Long): String {
        return db.rawQuery("SELECT title FROM conversations WHERE id=?", arrayOf(conversationId)).use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) ?: "未命名对话" else "未命名对话"
        }
    }

    fun loadMessages(conversationId: Long): List<MessageView> {
        val sql = """
            SELECT id, conversation_id, seq, role, content, thinking, model, created_ts,
                   files_json, extras_json
            FROM messages WHERE conversation_id=? ORDER BY seq ASC
        """.trimIndent()
        return db.rawQuery(sql, arrayOf(conversationId)).use { cursor ->
            val result = mutableListOf<MessageView>()
            while (cursor.moveToNext()) {
                result += MessageView(
                    id = cursor.getLong(0),
                    conversationId = cursor.getLong(1),
                    seq = cursor.getInt(2),
                    role = cursor.getString(3) ?: "assistant",
                    content = cursor.getString(4) ?: "",
                    thinking = cursor.getString(5) ?: "",
                    model = cursor.getStringOrNull(6),
                    createdTs = cursor.getDoubleOrNull(7),
                    filesJson = cursor.getString(8) ?: "[]",
                    extrasJson = cursor.getString(9) ?: "[]",
                )
            }
            result
        }
    }

    fun dbInfo(): DbInfo {
        val version = db.rawQuery("SELECT sqlite_version()", null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) ?: "unknown" else "unknown"
        }
        val fts5 = try {
            db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS temp.fts5_probe USING fts5(x)")
            db.execSQL("DROP TABLE temp.fts5_probe")
            true
        } catch (_: Exception) {
            false
        }
        return DbInfo(version, fts5)
    }

    fun clearAll() {
        val path = dbFile.path
        try {
            db.close()
        } catch (_: Exception) {
        }
        SQLiteDatabase.deleteDatabase(dbFile)
        listOf("", "-wal", "-shm", "-journal").forEach { suffix ->
            val file = File(path + suffix)
            if (file.exists()) file.delete()
        }
        directory.mkdirs()
        db = openDatabase()
    }

    fun checkpoint() {
        try {
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
        } catch (_: Exception) {
        }
    }

    fun close() {
        try {
            checkpoint()
            db.close()
        } catch (_: Exception) {
        }
    }

    private fun count(sql: String): Int =
        db.rawQuery(sql, null).use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }

    private fun bindNullableString(statement: SQLiteStatement, index: Int, value: String?) {
        if (value == null) statement.bindNull(index) else statement.bindString(index, value)
    }

    private fun bindNullableDouble(statement: SQLiteStatement, index: Int, value: Double?) {
        if (value == null) statement.bindNull(index) else statement.bindDouble(index, value)
    }

    private fun Cursor.getStringOrNull(index: Int): String? = if (isNull(index)) null else getString(index)

    private fun Cursor.getDoubleOrNull(index: Int): Double? = if (isNull(index)) null else getDouble(index)

    companion object {
        private const val SCHEMA_VERSION = 4
    }
}

