package org.icebergarcheology.deepseekarchive.ui

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.text.method.LinkMovementMethod
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.icebergarcheology.deepseekarchive.ConversationDetail
import org.icebergarcheology.deepseekarchive.ProbeUiState
import org.icebergarcheology.deepseekarchive.importer.ProbeImporter
import org.icebergarcheology.deepseekarchive.model.ConversationSummary
import org.icebergarcheology.deepseekarchive.model.ImportPhase
import org.icebergarcheology.deepseekarchive.model.ImportState
import org.icebergarcheology.deepseekarchive.model.MessageView
import org.icebergarcheology.deepseekarchive.model.SearchHit
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.noties.markwon.Markwon
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.ext.tables.TablePlugin

private const val APP_VERSION = "0.3.0-probe"
private const val SIGNATURE = "注释及开发者：Iceberg Archaeology Project · icebergdaizhihua"
private const val COPYRIGHT = "软件著作权：© 2026 Iceberg Archaeology Project · icebergdaizhihua · @Xu QunYi"
private const val HARD_LIMIT = 5L * 1024L * 1024L * 1024L

@Composable
fun ProbeScreen(
    state: ProbeUiState,
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onImportTree: () -> Unit,
    onImportFiles: () -> Unit,
    onCancelImport: () -> Unit,
    onQueryChange: (String) -> Unit,
    onOpenConversation: (Long) -> Unit,
    onCloseConversation: () -> Unit,
    onClearArchive: () -> Unit,
    onRequestDiagnostics: ((String) -> Unit) -> Unit,
    onExportDiagnostics: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var showClearDialog by remember { mutableStateOf(false) }
    var diagnosticsText by remember { mutableStateOf<String?>(null) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    val running = state.importState.phase == ImportPhase.RUNNING
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    fun closeDrawer() {
        scope.launch { drawerState.close() }
    }

    if (state.detail != null) {
        ConversationDialog(detail = state.detail, onClose = onCloseConversation)
    }
    if (showDiagnostics && diagnosticsText != null) {
        DiagnosticsDialog(
            report = diagnosticsText.orEmpty(),
            onClose = { showDiagnostics = false },
            onExport = {
                showDiagnostics = false
                onExportDiagnostics(diagnosticsText.orEmpty())
            },
        )
    }
    if (showAbout) {
        AboutDialog(onClose = { showAbout = false })
    }
    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = colors.background,
            titleContentColor = colors.onBackground,
            textContentColor = colors.onBackground,
            title = { Text("清空资料库", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "将删除应用私有目录中的全部账号、会话、消息和搜索索引。原始 JSON 文件不会被修改。是否继续？",
                    color = colors.onBackground,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearDialog = false
                    onClearArchive()
                }) { Text("清空", color = colors.onBackground, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("取消", color = colors.onBackground)
                }
            },
        )
    }

    val requestDiagnostics = {
        onRequestDiagnostics { report ->
            diagnosticsText = report
            showDiagnostics = true
        }
        Unit
    }
    val canClear = !running && state.stats.totalBytes > 0

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val wideLayout = maxWidth >= 720.dp
        if (wideLayout) {
            Row(modifier = Modifier.fillMaxSize()) {
                Surface(
                    modifier = Modifier
                        .width(262.dp)
                        .fillMaxHeight(),
                    color = colors.background,
                ) {
                    SidebarContent(
                        darkTheme = darkTheme,
                        canClear = canClear,
                        onToggleTheme = onToggleTheme,
                        onHome = {},
                        onDiagnostics = requestDiagnostics,
                        onAbout = { showAbout = true },
                        onClear = { showClearDialog = true },
                    )
                }
                VerticalDivider(color = colors.outline)
                Box(modifier = Modifier.weight(1f)) {
                    ProbeMainContent(
                        state = state,
                        darkTheme = darkTheme,
                        running = running,
                        onToggleTheme = onToggleTheme,
                        onImportTree = onImportTree,
                        onImportFiles = onImportFiles,
                        onCancelImport = onCancelImport,
                        onQueryChange = onQueryChange,
                        onOpenConversation = onOpenConversation,
                        onDiagnostics = requestDiagnostics,
                        onAskClear = { showClearDialog = true },
                        showMenuButton = false,
                        onOpenMenu = {},
                    )
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        modifier = Modifier
                            .width(286.dp)
                            .fillMaxHeight(),
                        drawerContainerColor = colors.background,
                        drawerContentColor = colors.onBackground,
                        drawerShape = RectangleShape,
                    ) {
                        SidebarContent(
                            darkTheme = darkTheme,
                            canClear = canClear,
                            onToggleTheme = {
                                closeDrawer()
                                onToggleTheme()
                            },
                            onHome = ::closeDrawer,
                            onDiagnostics = {
                                closeDrawer()
                                requestDiagnostics()
                            },
                            onAbout = {
                                closeDrawer()
                                showAbout = true
                            },
                            onClear = {
                                closeDrawer()
                                showClearDialog = true
                            },
                        )
                    }
                },
            ) {
                ProbeMainContent(
                    state = state,
                    darkTheme = darkTheme,
                    running = running,
                    onToggleTheme = onToggleTheme,
                    onImportTree = onImportTree,
                    onImportFiles = onImportFiles,
                    onCancelImport = onCancelImport,
                    onQueryChange = onQueryChange,
                    onOpenConversation = onOpenConversation,
                    onDiagnostics = requestDiagnostics,
                    onAskClear = { showClearDialog = true },
                    showMenuButton = true,
                    onOpenMenu = { scope.launch { drawerState.open() } },
                )
            }
        }
    }
}

@Composable
private fun ProbeMainContent(
    state: ProbeUiState,
    darkTheme: Boolean,
    running: Boolean,
    onToggleTheme: () -> Unit,
    onImportTree: () -> Unit,
    onImportFiles: () -> Unit,
    onCancelImport: () -> Unit,
    onQueryChange: (String) -> Unit,
    onOpenConversation: (Long) -> Unit,
    onDiagnostics: () -> Unit,
    onAskClear: () -> Unit,
    showMenuButton: Boolean,
    onOpenMenu: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Scaffold(
        containerColor = colors.background,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { scaffoldPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(scaffoldPadding),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 28.dp),
        ) {
            item {
                Header(
                    darkTheme = darkTheme,
                    onToggleTheme = onToggleTheme,
                    showMenuButton = showMenuButton,
                    onOpenMenu = onOpenMenu,
                )
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = colors.outline)
            }
            item {
                SectionTitle("导入 DeepSeek 导出数据", "流式解析 · 原始 JSON 只读 · 无网络权限")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MonoButton(
                        text = "选择导出文件夹",
                        onClick = onImportTree,
                        primary = true,
                        enabled = !running,
                        modifier = Modifier.weight(1f),
                    )
                    MonoButton(
                        text = "选择 JSON 文件",
                        onClick = onImportFiles,
                        primary = false,
                        enabled = !running,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(12.dp))
                ImportStatusCard(state.importState, onCancelImport = onCancelImport)
                Spacer(Modifier.height(12.dp))
                ArchiveSummary(state)
                Spacer(Modifier.height(22.dp))
                HorizontalDivider(color = colors.outline)
            }
            item {
                SectionTitle("搜索资料库", "中文 bigram + 英文词元 · FTS5")
                SearchField(state.query, onQueryChange)
                Spacer(Modifier.height(8.dp))
                SearchMeta(state)
                Spacer(Modifier.height(4.dp))
            }

            if (state.query.isBlank()) {
                if (state.recent.isEmpty()) {
                    item {
                        EmptyHint(
                            if (running) "导入进行中，完成后会话会显示在这里。" else "还没有会话。选择 DeepSeek 导出文件夹开始导入。"
                        )
                    }
                } else {
                    item { SubTitle("最近会话 · ${state.recent.size}") }
                    items(state.recent, key = { "recent-${it.id}" }) { conversation ->
                        RecentConversationRow(conversation, onClick = { onOpenConversation(conversation.id) })
                    }
                }
            } else if (state.search.error != null) {
                item { ErrorHint(state.search.error) }
            } else if (!state.searching && state.search.hits.isEmpty() && state.search.query.isNotBlank()) {
                item { EmptyHint("没有找到匹配内容。可以尝试更短的中文关键词或使用 OR。") }
            } else {
                items(state.search.hits, key = { "hit-${it.messageId}-${it.conversationId}" }) { hit ->
                    SearchHitRow(hit, onClick = { onOpenConversation(hit.conversationId) })
                }
            }

            item {
                Spacer(Modifier.height(22.dp))
                HorizontalDivider(color = colors.outline)
                SectionTitle("资料库与诊断", "所有私有数据均可在应用内删除")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MonoButton(
                        text = "查看诊断与性能",
                        onClick = onDiagnostics,
                        enabled = true,
                        modifier = Modifier.weight(1f),
                    )
                    MonoButton(
                        text = "清空资料库",
                        onClick = onAskClear,
                        enabled = !running && state.stats.totalBytes > 0,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "资料库达到 5GB 硬上限时会停止继续导入；已提交数据仍可搜索或清空。卸载应用会由系统删除全部私有数据。",
                    color = colors.onBackground.copy(alpha = 0.68f),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
                Spacer(Modifier.height(24.dp))
                HorizontalDivider(color = colors.outline)
                Text(
                    SIGNATURE,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp),
                    color = colors.onBackground.copy(alpha = 0.65f),
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                )
                Text(
                    COPYRIGHT,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    color = colors.onBackground.copy(alpha = 0.65f),
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                )
            }
        }
    }
}

@Composable
private fun Header(
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    showMenuButton: Boolean,
    onOpenMenu: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showMenuButton) {
            MonoButton(
                text = "菜单",
                onClick = onOpenMenu,
                enabled = true,
                compact = true,
            )
            Spacer(Modifier.width(10.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "DeepSeek Archive",
                color = colors.onBackground,
                fontSize = 26.sp,
                lineHeight = 31.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "Android ImportProbe $APP_VERSION · 64-bit arm64",
                modifier = Modifier.padding(top = 3.dp),
                color = colors.onBackground.copy(alpha = 0.65f),
                fontSize = 12.sp,
            )
        }
        Spacer(Modifier.width(10.dp))
        MonoButton(
            text = if (darkTheme) "切到白底" else "切到黑底",
            onClick = onToggleTheme,
            primary = false,
            enabled = true,
            compact = true,
        )
    }
}

@Composable
private fun SidebarContent(
    darkTheme: Boolean,
    canClear: Boolean,
    onToggleTheme: () -> Unit,
    onHome: () -> Unit,
    onDiagnostics: () -> Unit,
    onAbout: () -> Unit,
    onClear: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 18.dp),
    ) {
        Text(
            "DeepSeek Archive",
            color = colors.onBackground,
            fontSize = 21.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            "Android $APP_VERSION",
            modifier = Modifier.padding(top = 2.dp),
            color = colors.onBackground.copy(alpha = 0.6f),
            fontSize = 11.sp,
        )
        Spacer(Modifier.height(15.dp))
        HorizontalDivider(color = colors.outline)
        Spacer(Modifier.height(11.dp))
        SidebarNavItem(
            title = "资料库与搜索",
            subtitle = "导入 · 搜索 · 阅读",
            selected = true,
            enabled = true,
            onClick = onHome,
        )
        SidebarNavItem(
            title = "诊断与性能",
            subtitle = "设备 · 内存 · 耗时",
            selected = false,
            enabled = true,
            onClick = onDiagnostics,
        )
        SidebarNavItem(
            title = "关于与著作权",
            subtitle = "版本 · 署名 · 隐私",
            selected = false,
            enabled = true,
            onClick = onAbout,
        )
        SidebarNavItem(
            title = if (darkTheme) "切换到白底黑字" else "切换到黑底白字",
            subtitle = "单一黑白主题",
            selected = false,
            enabled = true,
            onClick = onToggleTheme,
        )
        SidebarNavItem(
            title = "清空资料库",
            subtitle = "删除私有索引，不动原 JSON",
            selected = false,
            enabled = canClear,
            onClick = onClear,
        )
        Spacer(Modifier.weight(1f))
        HorizontalDivider(color = colors.outline)
        Text(
            "离线 · 无网络权限 · 5GB 上限",
            modifier = Modifier.padding(top = 12.dp),
            color = colors.onBackground.copy(alpha = 0.58f),
            fontSize = 10.sp,
        )
        Text(
            SIGNATURE,
            modifier = Modifier.padding(top = 7.dp),
            color = colors.onBackground.copy(alpha = 0.7f),
            fontSize = 10.sp,
            lineHeight = 15.sp,
        )
        Text(
            COPYRIGHT,
            modifier = Modifier.padding(top = 4.dp),
            color = colors.onBackground.copy(alpha = 0.7f),
            fontSize = 10.sp,
            lineHeight = 15.sp,
        )
    }
}

@Composable
private fun SidebarNavItem(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val background = if (selected) colors.onBackground else Color.Transparent
    val foreground = when {
        !enabled -> colors.onBackground.copy(alpha = 0.32f)
        selected -> colors.background
        else -> colors.onBackground
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .background(background)
            .border(1.dp, if (selected) background else colors.outlineVariant)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            title,
            color = foreground,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            subtitle,
            modifier = Modifier.padding(top = 2.dp),
            color = if (selected) foreground.copy(alpha = 0.72f) else foreground.copy(alpha = 0.58f),
            fontSize = 10.sp,
        )
    }
}

@Composable
private fun AboutDialog(onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = colors.background,
        titleContentColor = colors.onBackground,
        textContentColor = colors.onBackground,
        title = { Text("关于与著作权", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("DeepSeek Archive Android", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(
                    "版本 $APP_VERSION · 64-bit arm64",
                    modifier = Modifier.padding(top = 3.dp),
                    color = colors.onBackground.copy(alpha = 0.62f),
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(14.dp))
                Text("软件著作权与署名", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(
                    COPYRIGHT,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 7.dp)
                        .border(1.dp, colors.onBackground.copy(alpha = 0.65f))
                        .padding(11.dp),
                    color = colors.onBackground,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    SIGNATURE,
                    modifier = Modifier.padding(top = 9.dp),
                    color = colors.onBackground.copy(alpha = 0.75f),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
                Text(
                    "本软件为离线聊天记录阅读与检索工具。不联网、不登录账号、不修改原始 JSON。数据保存在应用私有目录，可在侧边栏或本页功能中清空。",
                    modifier = Modifier.padding(top = 13.dp),
                    color = colors.onBackground.copy(alpha = 0.7f),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) {
                Text("关闭", color = colors.onBackground, fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = Modifier.padding(top = 18.dp, bottom = 10.dp)) {
        Text(title, color = colors.onBackground, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(
            subtitle,
            modifier = Modifier.padding(top = 2.dp),
            color = colors.onBackground.copy(alpha = 0.62f),
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun SubTitle(text: String) {
    val colors = MaterialTheme.colorScheme
    Text(
        text,
        modifier = Modifier.padding(top = 12.dp, bottom = 5.dp),
        color = colors.onBackground.copy(alpha = 0.65f),
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun MonoButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    compact: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val filled = primary && enabled
    val background = if (filled) colors.onBackground else Color.Transparent
    val foreground = when {
        !enabled -> colors.onBackground.copy(alpha = 0.34f)
        filled -> colors.background
        else -> colors.onBackground
    }
    Box(
        modifier = modifier
            .background(background)
            .border(1.dp, if (enabled) colors.onBackground.copy(alpha = 0.75f) else colors.outline)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = if (compact) 11.dp else 12.dp, vertical = if (compact) 8.dp else 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = foreground,
            fontSize = if (compact) 12.sp else 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun ImportStatusCard(state: ImportState, onCancelImport: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, colors.outline)
            .padding(13.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(
                        when (state.phase) {
                            ImportPhase.RUNNING -> colors.onBackground
                            ImportPhase.DONE -> colors.onBackground
                            ImportPhase.ERROR -> colors.error
                            else -> colors.outline
                        }
                    )
            )
            Spacer(Modifier.width(8.dp))
            Text(
                when (state.phase) {
                    ImportPhase.IDLE -> "等待导入"
                    ImportPhase.RUNNING -> "正在导入与建立索引"
                    ImportPhase.DONE -> "导入完成"
                    ImportPhase.CANCELLED -> "导入已取消"
                    ImportPhase.ERROR -> "导入中断"
                },
                color = if (state.phase == ImportPhase.ERROR) colors.error else colors.onBackground,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
            )
        }
        Text(
            state.message,
            modifier = Modifier.padding(top = 7.dp),
            color = colors.onBackground,
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
        if (state.phase == ImportPhase.RUNNING) {
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = colors.onBackground,
                trackColor = colors.outlineVariant,
            )
            if (state.sourceTotal > 0) {
                Text(
                    "数据源 ${state.sourceIndex}/${state.sourceTotal} · ${state.currentName}",
                    modifier = Modifier.padding(top = 7.dp),
                    color = colors.onBackground.copy(alpha = 0.62f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(9.dp))
            MonoButton("取消导入", onCancelImport, enabled = true, compact = true)
        } else if (state.phase != ImportPhase.IDLE) {
            Spacer(Modifier.height(7.dp))
            Text(
                "新增 ${state.imported} · 更新 ${state.updated} · 跳过 ${state.skipped} · 消息 ${state.messages}",
                color = colors.onBackground.copy(alpha = 0.7f),
                fontSize = 11.sp,
            )
            Text(
                "耗时 ${formatDuration(state.elapsedMs)} · 峰值 PSS ${"%.1f".format(Locale.ROOT, state.peakPssMb)} MB · 输入 ${ProbeImporter.formatBytes(state.sourceBytes)}",
                modifier = Modifier.padding(top = 3.dp),
                color = colors.onBackground.copy(alpha = 0.7f),
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun ArchiveSummary(state: ProbeUiState) {
    val colors = MaterialTheme.colorScheme
    val stats = state.stats
    val fraction = (stats.totalBytes.toDouble() / HARD_LIMIT.toDouble()).coerceIn(0.0, 1.0).toFloat()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, colors.outline)
            .padding(13.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${stats.accounts} 个账号 · ${stats.conversations} 个对话 · ${stats.messages} 条消息",
                modifier = Modifier.weight(1f),
                color = colors.onBackground,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "${ProbeImporter.formatBytes(stats.totalBytes)} / 5.0 GB",
                color = colors.onBackground.copy(alpha = 0.65f),
                fontSize = 11.sp,
            )
        }
        Spacer(Modifier.height(9.dp))
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp),
            color = colors.onBackground,
            trackColor = colors.outlineVariant,
        )
        val accountLine = state.accounts.joinToString("  ·  ") { account ->
            val detail = account.mobile?.let { org.icebergarcheology.deepseekarchive.parser.TextTokens.maskMobile(it) }
                ?: account.email
                ?: account.provider
            if (detail.isNullOrBlank()) account.displayName else "${account.displayName} ($detail)"
        }
        if (accountLine.isNotBlank()) {
            Text(
                accountLine,
                modifier = Modifier.padding(top = 7.dp),
                color = colors.onBackground.copy(alpha = 0.62f),
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        textStyle = TextStyle(
            color = colors.onBackground,
            fontSize = 16.sp,
            lineHeight = 22.sp,
        ),
        cursorBrush = SolidColor(colors.onBackground),
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, colors.onBackground.copy(alpha = 0.62f))
                    .padding(horizontal = 13.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        "搜索关键词，例如：历史数据",
                        color = colors.onBackground.copy(alpha = 0.42f),
                        fontSize = 15.sp,
                    )
                }
                inner()
            }
        },
    )
}

@Composable
private fun SearchMeta(state: ProbeUiState) {
    val colors = MaterialTheme.colorScheme
    val text = when {
        state.query.isBlank() -> "输入后自动搜索；多个词为 AND，使用 OR 或 | 可扩大范围。"
        state.searching -> "正在搜索…"
        state.search.error != null -> state.search.error
        else -> "${state.search.elapsedMs.roundToInt()} ms · 命中 ${state.search.hits.size} 条${if (state.search.hasMore) "及以上" else ""}"
    }
    Text(
        text,
        color = if (state.search.error != null) colors.error else colors.onBackground.copy(alpha = 0.65f),
        fontSize = 11.sp,
    )
}

@Composable
private fun RecentConversationRow(conversation: ConversationSummary, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 11.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!conversation.isRead) {
                Box(Modifier.size(6.dp).background(colors.onBackground))
                Spacer(Modifier.width(7.dp))
            }
            Text(
                conversation.title,
                modifier = Modifier.weight(1f),
                color = colors.onBackground,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                formatDate(conversation.updatedTs),
                color = colors.onBackground.copy(alpha = 0.55f),
                fontSize = 11.sp,
            )
        }
        Text(
            "${conversation.messageCount} 条消息 · ${conversation.model ?: "未知模型"}",
            modifier = Modifier.padding(top = 4.dp),
            color = colors.onBackground.copy(alpha = 0.62f),
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(1.dp))
        HorizontalDivider(color = colors.outlineVariant)
    }
}

@Composable
private fun SearchHitRow(hit: SearchHit, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val badge = when (hit.role) {
        "user" -> "你"
        "title" -> "标题"
        "system" -> "系统"
        else -> "答"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 11.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                " $badge ",
                modifier = Modifier.border(1.dp, colors.onBackground.copy(alpha = 0.6f)),
                color = colors.onBackground,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(7.dp))
            Text(
                hit.conversationTitle,
                modifier = Modifier.weight(1f),
                color = colors.onBackground,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                formatDate(hit.createdTs),
                color = colors.onBackground.copy(alpha = 0.55f),
                fontSize = 10.sp,
            )
        }
        Text(
            hit.snippet,
            modifier = Modifier.padding(top = 7.dp),
            color = colors.onBackground.copy(alpha = 0.86f),
            fontSize = 13.sp,
            lineHeight = 19.sp,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
        val details = buildList {
            if (hit.seq >= 0) add("第 ${hit.seq + 1} 条")
            hit.model?.takeIf { it.isNotBlank() }?.let(::add)
            if (hit.hasThinking) add("含思考过程")
        }.joinToString(" · ")
        if (details.isNotBlank()) {
            Text(
                details,
                modifier = Modifier.padding(top = 4.dp),
                color = colors.onBackground.copy(alpha = 0.55f),
                fontSize = 11.sp,
            )
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = colors.outlineVariant)
    }
}

@Composable
private fun EmptyHint(text: String) {
    val colors = MaterialTheme.colorScheme
    Text(
        text,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, colors.outline)
            .padding(14.dp),
        color = colors.onBackground.copy(alpha = 0.68f),
        fontSize = 13.sp,
        lineHeight = 20.sp,
    )
}

@Composable
private fun ErrorHint(text: String) {
    val colors = MaterialTheme.colorScheme
    Text(
        text,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, colors.error)
            .padding(14.dp),
        color = colors.error,
        fontSize = 13.sp,
        lineHeight = 20.sp,
    )
}

@Composable
private fun ConversationDialog(detail: ConversationDetail, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            color = colors.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            detail.title,
                            color = colors.onBackground,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${detail.messages.size} 条消息 · ImportProbe 纯文本阅读",
                            color = colors.onBackground.copy(alpha = 0.6f),
                            fontSize = 11.sp,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    MonoButton("关闭", onClose, enabled = true, compact = true)
                }
                HorizontalDivider(color = colors.outline)
                if (detail.messages.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("此会话没有可显示的消息", color = colors.onBackground)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                    ) {
                        items(detail.messages, key = { it.id }) { message ->
                            MessageBlock(message)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageBlock(message: MessageView) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    var showThinking by remember(message.id) { mutableStateOf(false) }
    var previewImage by remember(message.id) { mutableStateOf<AttachmentInfo?>(null) }
    var previewFile by remember(message.id) { mutableStateOf<AttachmentInfo?>(null) }
    val attachments = remember(message.filesJson) { parseAttachments(message.filesJson) }
    val extras = remember(message.extrasJson) { parseExtras(message.extrasJson) }
    val role = when (message.role) {
        "user" -> "你"
        "assistant" -> message.model ?: "DeepSeek"
        "system" -> "系统"
        "tool" -> "工具"
        else -> message.role
    }
    previewImage?.let { attachment ->
        ImageAttachmentDialog(attachment = attachment, onClose = { previewImage = null })
    }
    previewFile?.let { attachment ->
        FileAttachmentDialog(
            attachment = attachment,
            onClose = { previewFile = null },
            onOpenExternal = { openAttachmentExternally(context, attachment) },
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 11.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                role,
                color = colors.onBackground,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                formatDate(message.createdTs),
                color = colors.onBackground.copy(alpha = 0.56f),
                fontSize = 11.sp,
            )
        }
        if (message.thinking.isNotEmpty()) {
            Text(
                if (showThinking) "− 收起思考过程" else "+ 展开思考过程（${message.thinking.length} 字）",
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clickable { showThinking = !showThinking }
                    .border(1.dp, colors.outline)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                color = colors.onBackground.copy(alpha = 0.8f),
                fontSize = 11.sp,
            )
            if (showThinking) {
                MarkdownText(
                    markdown = message.thinking,
                    color = colors.onBackground.copy(alpha = 0.72f),
                    fontSize = 12.5f,
                    modifier = Modifier.padding(top = 7.dp),
                )
            }
        }
        if (message.content.isNotEmpty()) {
            MarkdownText(
                markdown = message.content,
                color = colors.onBackground,
                fontSize = 15f,
                modifier = Modifier.padding(top = 7.dp),
            )
        }
        if (attachments.isNotEmpty()) {
            Text(
                "附件 · ${attachments.size}",
                modifier = Modifier.padding(top = 12.dp),
                color = colors.onBackground.copy(alpha = 0.62f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
            attachments.forEach { attachment ->
                if (attachment.isImage && attachment.uri.isNotBlank()) {
                    InlineImageAttachment(attachment, onClick = { previewImage = attachment })
                } else {
                    AttachmentRow(attachment, onClick = { previewFile = attachment })
                }
            }
        }
        if (extras.isNotEmpty()) {
            extras.forEach { extra ->
                val title = if (extra.type.contains("search") || extra.type.contains("citation")) {
                    "联网搜索与引用"
                } else {
                    "工具记录"
                }
                Text(
                    title,
                    modifier = Modifier.padding(top = 11.dp),
                    color = colors.onBackground.copy(alpha = 0.62f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
                MarkdownText(
                    markdown = extra.content,
                    color = colors.onBackground.copy(alpha = 0.72f),
                    fontSize = 12.5f,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = colors.outlineVariant)
    }
}

@Composable
private fun MarkdownText(
    markdown: String,
    color: Color,
    fontSize: Float,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipped = remember(markdown) { clipForDisplay(markdown) }
    if (remember(clipped) { MarkdownUtils.containsMath(clipped) }) {
        FormulaWebView(
            markdown = clipped,
            color = color,
            fontSize = fontSize,
            modifier = modifier,
        )
        return
    }
    val markwon = remember(context) {
        Markwon.builder(context)
            .usePlugin(StrikethroughPlugin.create())
            .usePlugin(TablePlugin.create(context))
            .build()
    }
    val normalized = remember(clipped) { MarkdownUtils.normalizeMathDelimiters(clipped) }
    AndroidView(
        modifier = modifier.fillMaxWidth(),
        factory = { ctx ->
            TextView(ctx).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                setPadding(0, 0, 0, 0)
                setTextIsSelectable(true)
                movementMethod = LinkMovementMethod.getInstance()
            }
        },
        update = { textView ->
            textView.setTextColor(color.toArgb())
            textView.setLinkTextColor(color.toArgb())
            textView.textSize = fontSize
            textView.setLineSpacing(0f, 1.24f)
            markwon.setMarkdown(textView, normalized)
        },
    )
}

@Composable
private fun FormulaWebView(
    markdown: String,
    color: Color,
    fontSize: Float,
    modifier: Modifier = Modifier,
) {
    val html = remember(markdown, color, fontSize) {
        buildFormulaHtml(markdown, color, fontSize)
    }
    var heightDp by remember(markdown, color, fontSize) { mutableStateOf(72) }
    AndroidView(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp.dp),
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = false
                settings.allowFileAccess = true
                settings.allowContentAccess = false
                settings.blockNetworkLoads = true
                settings.builtInZoomControls = false
                settings.displayZoomControls = false
                settings.textZoom = 100
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        val renderTag = view.tag as? Int
                        view.postDelayed({
                            view.evaluateJavascript(
                                "(function(){return Math.ceil(Math.max(document.documentElement.scrollHeight,document.body.scrollHeight));})()"
                            ) { raw ->
                                if (renderTag != null && view.tag == renderTag) {
                                    val cssPx = raw?.trim('"')?.toDoubleOrNull() ?: return@evaluateJavascript
                                    heightDp = cssPx.toInt().coerceIn(36, 16000)
                                }
                            }
                        }, 35)
                    }
                }
                tag = ""
            }
        },
        update = { webView ->
            val renderTag = html.hashCode()
            if (webView.tag != renderTag) {
                webView.tag = renderTag
                webView.loadDataWithBaseURL(
                    "file:///android_asset/markdown/",
                    html,
                    "text/html",
                    "UTF-8",
                    null,
                )
            }
        },
        onRelease = { webView ->
            webView.stopLoading()
            webView.destroy()
        },
    )
}

private fun buildFormulaHtml(markdown: String, color: Color, fontSize: Float): String {
    val prepared = MarkdownUtils.prepareForWeb(markdown)
    val formulaJson = JSONArray()
    prepared.formulas.forEach { formula ->
        formulaJson.put(
            JSONObject()
                .put("token", formula.token)
                .put("tex", formula.tex)
                .put("block", formula.block)
        )
    }
    val cssColor = String.format(Locale.ROOT, "#%06X", color.toArgb() and 0xFFFFFF)
    val dark = color.luminance() < 0.5f
    val soft = if (dark) "rgba(255,255,255,.085)" else "rgba(0,0,0,.055)"
    val border = if (dark) "rgba(255,255,255,.22)" else "rgba(0,0,0,.18)"
    val sourceJson = JSONObject.quote(prepared.markdown)
    val formulaArray = formulaJson.toString()
    return """
        <!doctype html>
        <html><head>
        <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0">
        <link rel="stylesheet" href="katex/katex.min.css">
        <style>
        html,body{margin:0;padding:0;background:transparent;color:$cssColor;}
        body{font-family:-apple-system,BlinkMacSystemFont,"Noto Sans CJK SC","Microsoft YaHei",sans-serif;
             font-size:${fontSize}px;line-height:1.62;word-break:break-word;overflow-wrap:anywhere;}
        #content{width:100%;}
        p{margin:.52em 0;}
        h1,h2,h3,h4,h5,h6{margin:.9em 0 .45em;line-height:1.32;font-weight:700;}
        h1{font-size:1.55em} h2{font-size:1.35em} h3{font-size:1.18em} h4{font-size:1.05em}
        ul,ol{margin:.45em 0;padding-left:1.55em;} li{margin:.2em 0;}
        blockquote{margin:.65em 0;padding:.2em .75em;border-left:3px solid $border;opacity:.82;}
        code{font-family:monospace;background:$soft;border-radius:3px;padding:.08em .32em;font-size:.92em;}
        pre{background:$soft;border:1px solid $border;padding:10px 11px;overflow-x:auto;white-space:pre;line-height:1.45;}
        pre code{background:transparent;padding:0;}
        table{border-collapse:collapse;width:100%;margin:.7em 0;font-size:.92em;}
        th,td{border:1px solid $border;padding:5px 7px;text-align:left;vertical-align:top;}
        th{font-weight:700;background:$soft;}
        a{color:inherit;text-decoration:underline;}
        img{max-width:100%;height:auto;}
        hr{border:0;border-top:1px solid $border;margin:1em 0;}
        .math-block{margin:.72em 0;overflow-x:auto;overflow-y:hidden;text-align:center;padding:2px 0;}
        .katex-display{margin:.5em 0;overflow-x:auto;overflow-y:hidden;padding:2px 0;}
        </style></head>
        <body><div id="content"></div>
        <script src="katex/katex.min.js"></script>
        <script src="marked/marked.umd.js"></script>
        <script>
        (function(){
          const source=$sourceJson;
          const formulas=$formulaArray;
          let html=marked.parse(source,{gfm:true,breaks:false});
          const tpl=document.createElement('template');
          tpl.innerHTML=html;
          tpl.content.querySelectorAll('script,iframe,object,embed,link,meta,style').forEach(n=>n.remove());
          tpl.content.querySelectorAll('*').forEach(el=>{
            for(const attr of Array.from(el.attributes)){
              const name=attr.name.toLowerCase();
              const value=attr.value||'';
              if(name.startsWith('on') || ((name==='href'||name==='src') && /^\s*javascript:/i.test(value))){
                el.removeAttribute(attr.name);
              }
            }
          });
          html=tpl.innerHTML;
          for(const item of formulas){
            let rendered='';
            try{
              rendered=katex.renderToString(item.tex,{
                displayMode:item.block,throwOnError:false,strict:'ignore',trust:false,output:'html'
              });
            }catch(e){ rendered='<code></code>'; }
            if(item.block){
              const block='<div class="math-block">'+rendered+'</div>';
              html=html.split('<p>'+item.token+'</p>').join(block);
              html=html.split(item.token).join(block);
            }else{
              html=html.split(item.token).join(rendered);
            }
          }
          document.getElementById('content').innerHTML=html;
        })();
        </script></body></html>
    """.trimIndent()
}

private data class AttachmentInfo(
    val name: String,
    val type: String,
    val size: Long?,
    val exportPath: String,
    val uri: String,
    val isImage: Boolean,
)

private data class ExtraInfo(val type: String, val content: String)

private fun parseAttachments(json: String): List<AttachmentInfo> {
    if (json.isBlank() || json == "[]") return emptyList()
    return try {
        val array = JSONArray(json)
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val name = item.optString("name").ifBlank { "附件" }
                val type = item.optString("type").lowercase(Locale.ROOT)
                val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                val isImage = item.optBoolean("is_image", false) ||
                    type == "image" ||
                    extension in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif")
                add(
                    AttachmentInfo(
                        name = name,
                        type = type,
                        size = if (item.isNull("size")) null else item.optLong("size").takeIf { it > 0 },
                        exportPath = item.optString("export_path"),
                        uri = item.optString("uri"),
                        isImage = isImage,
                    )
                )
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

private fun parseExtras(json: String): List<ExtraInfo> {
    if (json.isBlank() || json == "[]") return emptyList()
    return try {
        val array = JSONArray(json)
        buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val content = item.optString("content").trim()
                if (content.isNotEmpty()) add(ExtraInfo(item.optString("type"), content))
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

@Composable
private fun InlineImageAttachment(attachment: AttachmentInfo, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue = null, attachment.uri) {
        value = withContext(Dispatchers.IO) {
            decodeSampledBitmap(context, Uri.parse(attachment.uri), 1600)
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .border(1.dp, colors.outline)
            .clickable(onClick = onClick)
            .padding(7.dp),
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!,
                contentDescription = attachment.name,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 80.dp, max = 320.dp),
                contentScale = ContentScale.Fit,
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("正在读取图片…", color = colors.onBackground.copy(alpha = 0.58f), fontSize = 12.sp)
            }
        }
        Text(
            attachment.name + attachment.size?.let { " · ${formatFileSize(it)}" }.orEmpty(),
            modifier = Modifier.padding(top = 5.dp, start = 2.dp, end = 2.dp),
            color = colors.onBackground.copy(alpha = 0.68f),
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AttachmentRow(attachment: AttachmentInfo, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val detail = buildList {
        add(if (attachment.isImage) "图片" else attachment.type.ifBlank { "文件" })
        attachment.size?.let { add(formatFileSize(it)) }
        if (attachment.uri.isBlank()) add("原导出未包含本体")
    }.joinToString(" · ")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .border(1.dp, colors.outline)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (attachment.isImage) "图片" else "文件",
            modifier = Modifier.border(1.dp, colors.onBackground.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 2.dp),
            color = colors.onBackground,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                attachment.name,
                color = colors.onBackground,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(detail, color = colors.onBackground.copy(alpha = 0.58f), fontSize = 10.sp)
        }
    }
}

@Composable
private fun ImageAttachmentDialog(attachment: AttachmentInfo, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue = null, attachment.uri) {
        value = withContext(Dispatchers.IO) {
            decodeSampledBitmap(context, Uri.parse(attachment.uri), 2400)
        }
    }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            color = colors.background,
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        attachment.name,
                        modifier = Modifier.weight(1f),
                        color = colors.onBackground,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(8.dp))
                    MonoButton("其他应用", { openAttachmentExternally(context, attachment) }, true, compact = true)
                    Spacer(Modifier.width(6.dp))
                    MonoButton("关闭", onClose, true, compact = true)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap!!,
                            contentDescription = attachment.name,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                        )
                    } else {
                        Text("正在加载图片…", color = colors.onBackground.copy(alpha = 0.65f))
                    }
                }
            }
        }
    }
}

private data class AttachmentTextState(
    val loading: Boolean = true,
    val text: String? = null,
)

@Composable
private fun FileAttachmentDialog(
    attachment: AttachmentInfo,
    onClose: () -> Unit,
    onOpenExternal: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val state by produceState(initialValue = AttachmentTextState(), attachment.uri) {
        value = if (attachment.uri.isBlank()) {
            AttachmentTextState(loading = false, text = null)
        } else {
            val text = withContext(Dispatchers.IO) {
                readTextAttachment(context, attachment)
            }
            AttachmentTextState(loading = false, text = text)
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = colors.background,
        titleContentColor = colors.onBackground,
        textContentColor = colors.onBackground,
        title = {
            Text(
                attachment.name,
                fontWeight = FontWeight.Bold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column {
                val meta = buildList {
                    add(attachment.type.ifBlank { "文件" })
                    attachment.size?.let { add(formatFileSize(it)) }
                    if (attachment.exportPath.isNotBlank()) add(attachment.exportPath)
                }.joinToString("\n")
                Text(meta, color = colors.onBackground.copy(alpha = 0.62f), fontSize = 11.sp, lineHeight = 16.sp)
                Spacer(Modifier.height(10.dp))
                when {
                    state.loading -> Text("正在读取文件…", color = colors.onBackground)
                    state.text != null -> SelectionContainer {
                        Text(
                            state.text.orEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 430.dp)
                                .verticalScroll(rememberScrollState()),
                            color = colors.onBackground,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    attachment.uri.isBlank() -> Text(
                        "原导出目录没有包含这个文件的本体（export_path 为空），只能保留文件名和元数据。",
                        color = colors.onBackground.copy(alpha = 0.78f),
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    )
                    else -> Text(
                        "该文件不是可预览的纯文本。可尝试使用其他应用打开。",
                        color = colors.onBackground.copy(alpha = 0.78f),
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    )
                }
            }
        },
        confirmButton = {
            Row {
                if (attachment.uri.isNotBlank()) {
                    TextButton(onClick = onOpenExternal) {
                        Text("其他应用打开", color = colors.onBackground, fontWeight = FontWeight.Bold)
                    }
                }
                TextButton(onClick = onClose) {
                    Text("关闭", color = colors.onBackground, fontWeight = FontWeight.Bold)
                }
            }
        },
    )
}

private fun clipForDisplay(value: String): String {
    val limit = 60_000
    return if (value.length <= limit) value else value.take(limit) + "\n\n[3.0 仅显示前 60,000 字；索引与数据库保留全文]"
}

private fun decodeSampledBitmap(
    context: Context,
    uri: Uri,
    maxDimension: Int,
): androidx.compose.ui.graphics.ImageBitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)?.asImageBitmap()
        }
    } catch (_: Exception) {
        null
    }
}

private fun readTextAttachment(context: Context, attachment: AttachmentInfo): String? {
    val extension = attachment.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val textual = attachment.type.startsWith("text/") ||
        extension in setOf("txt", "md", "markdown", "json", "jsonl", "csv", "xml", "log", "yaml", "yml")
    if (!textual && attachment.type !in setOf("text", "")) return null
    return try {
        context.contentResolver.openInputStream(Uri.parse(attachment.uri))?.use { input ->
            val maxBytes = 256 * 1024
            val buffer = ByteArray(maxBytes)
            var total = 0
            while (total < maxBytes) {
                val read = input.read(buffer, total, maxBytes - total)
                if (read <= 0) break
                total += read
            }
            val text = String(buffer, 0, total, Charsets.UTF_8)
            if (total == maxBytes) text + "\n\n[仅预览前 256 KB]" else text
        }
    } catch (_: Exception) {
        null
    }
}

private fun openAttachmentExternally(context: Context, attachment: AttachmentInfo) {
    if (attachment.uri.isBlank()) return
    val extension = attachment.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val mime = when {
        attachment.type.contains("/") -> attachment.type
        extension in setOf("png") -> "image/png"
        extension in setOf("jpg", "jpeg") -> "image/jpeg"
        extension == "webp" -> "image/webp"
        extension == "gif" -> "image/gif"
        extension == "pdf" -> "application/pdf"
        else -> "*/*"
    }
    try {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(attachment.uri), mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, "没有可打开此文件的应用，或导出授权已失效", Toast.LENGTH_SHORT).show()
    }
}

private fun formatFileSize(bytes: Long): String {
    var value = bytes.toDouble()
    for (unit in listOf("B", "KB", "MB", "GB")) {
        if (value < 1024.0 || unit == "GB") {
            return if (unit == "B") "${value.toLong()} B" else String.format(Locale.ROOT, "%.1f %s", value, unit)
        }
        value /= 1024.0
    }
    return "$bytes B"
}

@Composable
private fun DiagnosticsDialog(report: String, onClose: () -> Unit, onExport: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            color = colors.background,
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "设备与性能诊断",
                        modifier = Modifier.weight(1f),
                        color = colors.onBackground,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    MonoButton("关闭", onClose, enabled = true, compact = true)
                }
                Text(
                    "报告不包含聊天正文、账号名称或标题。",
                    modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                    color = colors.onBackground.copy(alpha = 0.62f),
                    fontSize = 12.sp,
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .border(1.dp, colors.outline)
                ) {
                    SelectionContainer {
                        Text(
                            report,
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                            color = colors.onBackground,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                MonoButton(
                    "导出诊断 JSON",
                    onClick = onExport,
                    primary = true,
                    enabled = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private fun formatDate(timestamp: Double?): String {
    if (timestamp == null) return "时间未知"
    return try {
        Instant.ofEpochSecond(timestamp.toLong())
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    } catch (_: Exception) {
        "时间未知"
    }
}

private fun formatDuration(ms: Long): String {
    return if (ms < 1000) "${ms} ms" else String.format(Locale.ROOT, "%.1f s", ms / 1000.0)
}

