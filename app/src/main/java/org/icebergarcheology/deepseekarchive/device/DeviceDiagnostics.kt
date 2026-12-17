package org.icebergarcheology.deepseekarchive.device

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.StatFs
import androidx.core.content.ContextCompat
import org.icebergarcheology.deepseekarchive.data.ArchiveDatabase
import org.icebergarcheology.deepseekarchive.model.ImportState
import org.icebergarcheology.deepseekarchive.model.SearchResponse
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant

object DeviceDiagnostics {
    fun buildReport(
        context: Context,
        db: ArchiveDatabase,
        importState: ImportState,
        lastSearch: SearchResponse?,
    ): String {
        val stats = db.archiveStats()
        val dbInfo = db.dbInfo()
        val runtime = Runtime.getRuntime()
        val activityManager = ContextCompat.getSystemService(context, ActivityManager::class.java)
        val stat = StatFs(context.filesDir.absolutePath)
        val packageInfo = try {
            context.packageManager.getPackageInfo(context.packageName, 0)
        } catch (_: Exception) {
            null
        }
        val memoryInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(memoryInfo)
        val root = JSONObject()
        root.put("generated_at", Instant.now().toString())
        root.put("app_version", packageInfo?.versionName ?: "unknown")
        root.put("android_release", Build.VERSION.RELEASE)
        root.put("sdk_int", Build.VERSION.SDK_INT)
        root.put("security_patch", Build.VERSION.SECURITY_PATCH)
        root.put("manufacturer", Build.MANUFACTURER ?: "")
        root.put("model", Build.MODEL ?: "")
        root.put("device", Build.DEVICE ?: "")
        if (Build.VERSION.SDK_INT >= 31) root.put("soc_model", Build.SOC_MODEL)
        root.put("supported_abis", JSONArray(Build.SUPPORTED_ABIS.toList()))
        root.put("sqlite_version", dbInfo.sqliteVersion)
        root.put("fts5_available", dbInfo.fts5Available)
        root.put("runtime_max_mb", runtime.maxMemory() / 1024.0 / 1024.0)
        root.put("heap_limit_mb", activityManager?.memoryClass ?: 0)
        root.put("current_pss_mb", memoryInfo.totalPss / 1024.0)
        vmHwmMb()?.let { root.put("vm_hwm_mb", it) }
        root.put("app_files_total_gb", stat.totalBytes / 1024.0 / 1024.0 / 1024.0)
        root.put("app_files_free_gb", stat.availableBytes / 1024.0 / 1024.0 / 1024.0)
        root.put(
            "archive",
            JSONObject()
                .put("accounts", stats.accounts)
                .put("conversations", stats.conversations)
                .put("messages", stats.messages)
                .put("db_bytes", stats.dbBytes)
                .put("wal_bytes", stats.walBytes)
                .put("shm_bytes", stats.shmBytes)
                .put("total_bytes", stats.totalBytes)
                .put("hard_limit_bytes", 5L * 1024L * 1024L * 1024L)
        )
        root.put(
            "last_import",
            JSONObject()
                .put("phase", importState.phase.name)
                .put("source_bytes", importState.sourceBytes)
                .put("elapsed_ms", importState.elapsedMs)
                .put("imported", importState.imported)
                .put("updated", importState.updated)
                .put("skipped", importState.skipped)
                .put("messages", importState.messages)
                .put("peak_pss_mb", importState.peakPssMb)
                .put("error", importState.error ?: JSONObject.NULL)
        )
        if (lastSearch != null) {
            root.put(
                "last_search",
                JSONObject()
                    .put("elapsed_ms", lastSearch.elapsedMs)
                    .put("hits", lastSearch.hits.size)
                    .put("has_more", lastSearch.hasMore)
                    .put("error", lastSearch.error ?: JSONObject.NULL)
            )
        }
        return root.toString(2)
    }

    private fun vmHwmMb(): Double? {
        return try {
            val line = File("/proc/self/status").readLines().firstOrNull { it.startsWith("VmHWM:") } ?: return null
            val kb = Regex("(\\d+)").find(line)?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: return null
            kb / 1024.0
        } catch (_: Exception) {
            null
        }
    }
}

