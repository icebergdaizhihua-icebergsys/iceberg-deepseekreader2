package org.icebergarcheology.deepseekarchive.importer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.icebergarcheology.deepseekarchive.MainActivity
import org.icebergarcheology.deepseekarchive.R
import org.icebergarcheology.deepseekarchive.model.ImportPhase

class ImportService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                ImportCoordinator.requestCancel()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                if (job?.isActive == true) return START_NOT_STICKY
                val treeUris = intent.getStringArrayListExtra(EXTRA_TREE_URIS).orEmpty().map(Uri::parse)
                val fileUris = intent.getStringArrayListExtra(EXTRA_FILE_URIS).orEmpty().map(Uri::parse)
                startAsForeground()
                job = scope.launch {
                    try {
                        ProbeImporter.importUris(applicationContext, treeUris, fileUris)
                    } finally {
                        ServiceCompat.stopForeground(this@ImportService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startAsForeground() {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val cancelIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ImportService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_archive)
            .setContentTitle("DeepSeek Archive 正在导入")
            .setContentText("正在本机解析 JSON 并建立离线搜索索引")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "取消导入", cancelIntent)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun createChannel() {
        val manager = ContextCompat.getSystemService(this, NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "离线导入",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "DeepSeek Archive 本地数据导入进度"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "deepseek_archive_import"
        private const val NOTIFICATION_ID = 4101
        private const val ACTION_START = "org.icebergarcheology.deepseekarchive.action.START_IMPORT"
        private const val ACTION_CANCEL = "org.icebergarcheology.deepseekarchive.action.CANCEL_IMPORT"
        private const val EXTRA_TREE_URIS = "tree_uris"
        private const val EXTRA_FILE_URIS = "file_uris"

        fun start(context: Context, treeUris: List<Uri>, fileUris: List<Uri>) {
            val intent = Intent(context, ImportService::class.java)
                .setAction(ACTION_START)
                .putStringArrayListExtra(EXTRA_TREE_URIS, ArrayList(treeUris.map(Uri::toString)))
                .putStringArrayListExtra(EXTRA_FILE_URIS, ArrayList(fileUris.map(Uri::toString)))
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancel(context: Context) {
            context.startService(Intent(context, ImportService::class.java).setAction(ACTION_CANCEL))
        }
    }
}

