package org.icebergarcheology.deepseekarchive

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import org.icebergarcheology.deepseekarchive.importer.ImportService
import org.icebergarcheology.deepseekarchive.ui.ProbeScreen
import org.icebergarcheology.deepseekarchive.ui.theme.DeepSeekArchiveTheme

private data class PendingImport(
    val treeUris: List<Uri>,
    val fileUris: List<Uri>,
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val preferences = getSharedPreferences("archive_ui", Context.MODE_PRIVATE)
        setContent {
            ArchiveApp(preferences = preferences)
        }
    }

    @Composable
    private fun ArchiveApp(preferences: android.content.SharedPreferences) {
        val context = LocalContext.current
        val view = LocalView.current
        val viewModel: ProbeViewModel = viewModel()
        val state by viewModel.state.collectAsState()
        var darkTheme by rememberSaveable { mutableStateOf(preferences.getBoolean("dark_theme", false)) }
        var pendingImport by remember { mutableStateOf<PendingImport?>(null) }
        var pendingReport by remember { mutableStateOf<String?>(null) }

        SideEffect {
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }

        val notificationPermission = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) {
            pendingImport?.let { request ->
                ImportService.start(context, request.treeUris, request.fileUris)
            }
            pendingImport = null
        }

        fun beginImport(request: PendingImport) {
            val needsPermission = Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            if (needsPermission) {
                pendingImport = request
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                ImportService.start(context, request.treeUris, request.fileUris)
            }
        }

        val treePicker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocumentTree()
        ) { uri ->
            if (uri != null) {
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: SecurityException) {
                }
                beginImport(PendingImport(listOf(uri), emptyList()))
            }
        }

        val filePicker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenMultipleDocuments()
        ) { uris ->
            if (uris.isNotEmpty()) {
                uris.forEach { uri ->
                    try {
                        context.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (_: SecurityException) {
                    }
                }
                beginImport(PendingImport(emptyList(), uris))
            }
        }

        val diagnosticExporter = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            val report = pendingReport
            if (uri != null && report != null) {
                try {
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                        it.write(report)
                    }
                } catch (_: Exception) {
                }
            }
            pendingReport = null
        }

        DeepSeekArchiveTheme(darkTheme = darkTheme) {
            ProbeScreen(
                state = state,
                darkTheme = darkTheme,
                onToggleTheme = {
                    darkTheme = !darkTheme
                    preferences.edit { putBoolean("dark_theme", darkTheme) }
                },
                onImportTree = { treePicker.launch(null) },
                onImportFiles = {
                    filePicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                },
                onCancelImport = { ImportService.cancel(context) },
                onQueryChange = viewModel::onQueryChanged,
                onOpenConversation = viewModel::openConversation,
                onCloseConversation = viewModel::closeConversation,
                onClearArchive = viewModel::clearArchive,
                onRequestDiagnostics = viewModel::requestDiagnostics,
                onExportDiagnostics = { report ->
                    pendingReport = report
                    diagnosticExporter.launch("deepseek-archive-diagnostics.json")
                },
            )
        }
    }
}

