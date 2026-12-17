package org.icebergarcheology.deepseekarchive.importer

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Debug
import org.icebergarcheology.deepseekarchive.data.ArchiveDatabase
import org.icebergarcheology.deepseekarchive.model.ImportPhase
import org.icebergarcheology.deepseekarchive.model.ImportState
import org.icebergarcheology.deepseekarchive.model.ParsedConversation
import org.json.JSONArray
import java.io.File
import java.util.concurrent.TimeUnit

class ImportCancelledException : RuntimeException("用户取消导入")
class StorageQuotaExceededException : RuntimeException("资料库已达到 5GB 硬上限")

object ProbeImporter {
    const val HARD_LIMIT_BYTES = 5L * 1024L * 1024L * 1024L
    const val SOFT_LIMIT_BYTES = 45L * 1024L * 1024L * 1024L / 10L

    fun importUris(context: Context, treeUris: List<Uri>, fileUris: List<Uri>) {
        val started = System.nanoTime()
        val sources = mutableListOf<AccountSource>()
        try {
            treeUris.forEach { sources += SafSourceDiscovery.discoverTree(context, it) }
            fileUris.forEach { sources += SafSourceDiscovery.discoverSingleFile(context, it) }
            if (sources.isEmpty()) throw IllegalArgumentException("没有找到可导入的会话数据。")
        } catch (error: Exception) {
            ImportCoordinator.finish(
                ImportState(
                    phase = ImportPhase.ERROR,
                    message = "无法读取所选数据：${error.message ?: error.javaClass.simpleName}",
                    error = error.message ?: error.javaClass.simpleName,
                )
            )
            return
        }

        val sourceBytes = sources.sumOf { it.sourceBytes }
        ImportCoordinator.begin(
            totalSources = sources.size,
            sourceBytes = sourceBytes,
            message = "准备导入 ${sources.size} 个数据源…",
        )
        val db = ArchiveDatabase(context)
        var imported = 0
        var updated = 0
        var skipped = 0
        var messages = 0L
        var peakPss = 0.0
        var cancelled = false
        var accountIds = mutableSetOf<Long>()

        fun elapsedMs() = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        fun currentPssMb(): Double {
            return try {
                val info = Debug.MemoryInfo()
                Debug.getMemoryInfo(info)
                info.totalPss / 1024.0
            } catch (_: Exception) {
                0.0
            }
        }
        fun directoryBytes(): Long = db.directory.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L

        try {
            sources.forEachIndexed { index, source ->
                if (ImportCoordinator.isCancelRequested()) {
                    cancelled = true
                    return@forEachIndexed
                }
                val now = System.currentTimeMillis() / 1000.0
                val accountId = db.upsertAccount(source.profile, now)
                accountIds += accountId
                ImportCoordinator.source(
                    index + 1,
                    sources.size,
                    source.label,
                    "正在读取 ${source.profile.displayName} · ${source.label}",
                )
                val importedBefore = imported
                val updatedBefore = updated
                val skippedBefore = skipped
                val messagesBefore = messages
                val writer = db.ImportWriter(accountId)
                try {
                    val sessionUris = source.sessionUris.ifEmpty { listOf(source.conversationUri) }
                    for (sessionUri in sessionUris) {
                        if (ImportCoordinator.isCancelRequested()) throw ImportCancelledException()
                        val input = context.contentResolver.openInputStream(sessionUri)
                            ?: throw IllegalStateException("无法打开 ${source.label}")
                        input.use { stream ->
                            JsonStreamParser.parse(
                                stream,
                                onConversation = { rawConversation ->
                                    if (ImportCoordinator.isCancelRequested()) throw ImportCancelledException()
                                    val conversation = enrichAttachmentUris(rawConversation, source.attachmentUris)
                                    writer.write(conversation, sessionUri.toString(), now)
                                    imported = importedBefore + writer.imported
                                    updated = updatedBefore + writer.updated
                                    skipped = skippedBefore + writer.skipped
                                    messages = messagesBefore + writer.messageCount
                                    peakPss = maxOf(peakPss, currentPssMb())
                                    ImportCoordinator.progress(
                                        imported, updated, skipped, messages, elapsedMs(), peakPss
                                    )
                                    val bytes = directoryBytes()
                                    if (bytes >= HARD_LIMIT_BYTES) throw StorageQuotaExceededException()
                                },
                                onParsedObject = {
                                    if (ImportCoordinator.isCancelRequested()) throw ImportCancelledException()
                                    peakPss = maxOf(peakPss, currentPssMb())
                                    if (directoryBytes() >= HARD_LIMIT_BYTES) throw StorageQuotaExceededException()
                                },
                            )
                        }
                    }
                    writer.commit()
                } catch (_: ImportCancelledException) {
                    writer.commit()
                    cancelled = true
                } catch (_: StorageQuotaExceededException) {
                    writer.commit()
                    throw StorageQuotaExceededException()
                } finally {
                    imported = importedBefore + writer.imported
                    updated = updatedBefore + writer.updated
                    skipped = skippedBefore + writer.skipped
                    messages = messagesBefore + writer.messageCount
                    writer.close()
                }
                if (cancelled) return@forEachIndexed
                db.checkpoint()
                peakPss = maxOf(peakPss, currentPssMb())
                ImportCoordinator.progress(imported, updated, skipped, messages, elapsedMs(), peakPss)
            }
            db.checkpoint()
            val finalState = ImportState(
                phase = if (cancelled) ImportPhase.CANCELLED else ImportPhase.DONE,
                message = if (cancelled) {
                    "导入已安全停止，已提交批次保留"
                } else {
                    "导入完成：新增 $imported，更新 $updated，跳过 $skipped，索引 $messages 条消息"
                },
                sourceTotal = sources.size,
                imported = imported,
                updated = updated,
                skipped = skipped,
                messages = messages,
                sourceBytes = sourceBytes,
                elapsedMs = elapsedMs(),
                peakPssMb = peakPss,
            )
            ImportCoordinator.finish(finalState)
        } catch (error: StorageQuotaExceededException) {
            val size = directoryBytes()
            ImportCoordinator.finish(
                ImportState(
                    phase = ImportPhase.ERROR,
                    message = "已停止：资料库占用 ${formatBytes(size)}，达到 5GB 上限。已提交的数据仍可使用和删除。",
                    imported = imported,
                    updated = updated,
                    skipped = skipped,
                    messages = messages,
                    sourceBytes = sourceBytes,
                    elapsedMs = elapsedMs(),
                    peakPssMb = peakPss,
                    error = error.message,
                )
            )
        } catch (error: Exception) {
            ImportCoordinator.finish(
                ImportState(
                    phase = ImportPhase.ERROR,
                    message = "导入失败：${error.message ?: error.javaClass.simpleName}",
                    imported = imported,
                    updated = updated,
                    skipped = skipped,
                    messages = messages,
                    sourceBytes = sourceBytes,
                    elapsedMs = elapsedMs(),
                    peakPssMb = peakPss,
                    error = error.message ?: error.javaClass.simpleName,
                )
            )
        } finally {
            db.close()
        }
    }

    fun formatBytes(bytes: Long): String {
        var value = bytes.toDouble()
        for (unit in listOf("B", "KB", "MB", "GB", "TB")) {
            if (value < 1024.0 || unit == "TB") {
                return if (unit == "B") "${value.toLong()} B" else String.format(java.util.Locale.ROOT, "%.1f %s", value, unit)
            }
            value /= 1024.0
        }
        return "$bytes B"
    }

    private fun enrichAttachmentUris(
        conversation: ParsedConversation,
        attachmentUris: Map<String, String>,
    ): ParsedConversation {
        if (attachmentUris.isEmpty()) return conversation
        val updatedMessages = conversation.messages.map { message ->
            if (message.filesJson == "[]" || !message.filesJson.contains("export_path")) {
                return@map message
            }
            val files = try {
                JSONArray(message.filesJson)
            } catch (_: Exception) {
                return@map message
            }
            var changed = false
            for (index in 0 until files.length()) {
                val file = files.optJSONObject(index) ?: continue
                val exportPath = file.optString("export_path")
                    .replace('\\', '/')
                    .trimStart('/')
                    .removePrefix("./")
                if (exportPath.isBlank()) continue
                val uri = attachmentUris[exportPath]
                    ?: attachmentUris[exportPath.removePrefix("chat_sessions/")]
                if (!uri.isNullOrBlank()) {
                    file.put("uri", uri)
                    changed = true
                }
            }
            if (changed) message.copy(filesJson = files.toString()) else message
        }
        return conversation.copy(messages = updatedMessages)
    }
}

